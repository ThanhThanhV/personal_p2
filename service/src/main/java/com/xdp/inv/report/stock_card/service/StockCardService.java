package com.xdp.inv.report.stock_card.service;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.stock_card.dto.StockCardRequest;
import com.xdp.inv.report.stock_card.dto.StockCardResponse;
import com.xdp.inv.report.stock_card.dto.StockCardRow;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class StockCardService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final String OPENING = "OPENING";

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final ItemWarehouseHistoryRepo historyRepo;
    private final LotHistoryRepo lotHistoryRepo;
    private final ItemSiteHistoryRepo itemSiteHistoryRepo;
    private final ItemRepo itemRepo;
    private final SiteRepo siteRepo;
    private final InventoryReportService inventoryReportService;

    record SiteKey(Long itemId, Long siteId) {}

    @Transactional(readOnly = true)
    public List<StockCardResponse> search(RequestContext ctx, StockCardRequest request) {
        if (request == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.stock_card_report_request_required);
        if (request.getFromDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.stock_card_report_from_date_required);
        if (request.getToDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.stock_card_report_to_date_required);

        Long companyId = ctx.getCompanyId();

        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        // Step 1 — Resolve filters
        List<Site> allSites = siteRepo.findByCompanyId(companyId);

        List<Long> siteIds = new ArrayList<>();
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            allSites.stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(Site::getId)
                    .forEach(siteIds::add);
        } else {
            allSites.stream().map(Site::getId).forEach(siteIds::add);
        }

        List<Item> neededItems = itemRepo
                .findByCompanyIdAndCodeIn(companyId, new HashSet<>(request.getItemCodes()));

        if (neededItems.isEmpty()) return Collections.emptyList();

        List<Long> itemIds = neededItems.stream().map(Item::getId).collect(Collectors.toList());

        // Build itemInfoMap chỉ từ items cần thiết — không load toàn bộ company items
        Map<Long, ItemInfo> itemInfoMap = neededItems.stream().collect(Collectors.toMap(
                Item::getId,
                item -> new ItemInfo(
                        item.getCode(), item.getName(),
                        item.getUnit() != null ? item.getUnit() : "",
                        null, null,
                        item.getPricingMethod()
                )
        ));

        boolean siteIdsEmpty = siteIds.isEmpty();
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;

        // Step 2 — lastClosedMonth trước tháng fromDate
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate lastClosedMonth = monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);

        // Step 3 — summaryMap từ WarehouseMonthlySummary
        Map<SiteKey, BigDecimal> summaryMap = new HashMap<>();
        Instant gapStart;
        if (lastClosedMonth != null) {
            List<WarehouseMonthlySummary> summaryRows = monthlySummaryRepo.findClosingByMonthWithFilters(
                    companyId, lastClosedMonth,
                    List.of(0L), true,
                    itemIds, false
            );
            for (WarehouseMonthlySummary s : summaryRows) {
                if (!siteIdsEmpty && !siteIds.contains(s.getSiteId())) continue;
                SiteKey key = new SiteKey(s.getItemId(), s.getSiteId());
                summaryMap.merge(key, s.getClosingQty() != null ? s.getClosingQty() : ZERO, BigDecimal::add);
            }
            gapStart = lastClosedMonth.plusMonths(1).withDayOfMonth(1).atStartOfDay(VN_ZONE).toInstant();
        } else {
            gapStart = Instant.EPOCH;
        }

        // Step 4 — gapMap: net qty [gapStart, fromDate)
        Map<SiteKey, BigDecimal> gapMap = new HashMap<>();
        if (gapStart.isBefore(fromInstant)) {
            for (Object[] row : historyRepo.findNetQtyBySiteInRange(
                    companyId, gapStart, fromInstant, itemIds, false, safeSiteIds, siteIdsEmpty)) {
                SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                gapMap.merge(key, row[2] != null ? (BigDecimal) row[2] : ZERO, BigDecimal::add);
            }
        }

        // Step 5 — Phân loại AVERAGE / FIFO
        List<Long> averageItemIds = new ArrayList<>();
        List<Long> fifoItemIds = new ArrayList<>();
        for (Long id : itemIds) {
            ItemInfo info = itemInfoMap.get(id);
            if (info != null && ApplicationConstants.PricingMethod.MOVING_AVERAGE.name().equals(info.getPricingMethod())) {
                averageItemIds.add(id);
            } else {
                fifoItemIds.add(id);
            }
        }

        Set<Long> allSiteIdsSet = siteIdsEmpty
                ? allSites.stream().map(Site::getId).collect(Collectors.toSet())
                : new HashSet<>(siteIds);
        List<Long> allSiteIdsList = new ArrayList<>(allSiteIdsSet);

        // AVERAGE: WAC tại fromDate
        Map<String, BigDecimal> wacAtFrom = fetchAvgCost(companyId, fromInstant, averageItemIds, allSiteIdsList);

        // FIFO: net amount từ lot_history đến fromDate
        Map<SiteKey, BigDecimal> fifoOpeningGTMap = new HashMap<>();
        if (!fifoItemIds.isEmpty()) {
            for (Object[] row : lotHistoryRepo.findNetAmountBySiteUpTo(
                    companyId, fromInstant, fifoItemIds, false, safeSiteIds, siteIdsEmpty)) {
                SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                fifoOpeningGTMap.put(key, row[2] != null ? (BigDecimal) row[2] : ZERO);
            }
        }

        // Step 6 — Period transactions (CTE query)
        List<Object[]> txRows = historyRepo.findTransactionsBySiteInRange(
                companyId, fromInstant, toInstant, itemIds, false, safeSiteIds, siteIdsEmpty);

        // Group theo SiteKey, giữ thứ tự ORDER BY trong SQL
        Map<SiteKey, List<Object[]>> txByKey = new LinkedHashMap<>();
        for (Object[] row : txRows) {
            SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            txByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }
        // Thêm keys có opening nhưng không có giao dịch trong kỳ
        for (SiteKey key : summaryMap.keySet()) txByKey.putIfAbsent(key, Collections.emptyList());
        for (SiteKey key : gapMap.keySet()) txByKey.putIfAbsent(key, Collections.emptyList());

        // Master data
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> siteCodeMap = allSites.stream()
                .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));

        // Step 7 — Build response
        List<StockCardResponse> result = new ArrayList<>();

        for (Map.Entry<SiteKey, List<Object[]>> entry : txByKey.entrySet()) {
            SiteKey key = entry.getKey();
            List<Object[]> transactions = entry.getValue();

            BigDecimal openingSL = summaryMap.getOrDefault(key, ZERO).add(gapMap.getOrDefault(key, ZERO));
            boolean isAverage = averageItemIds.contains(key.itemId());
            BigDecimal openingGT = isAverage
                    ? openingSL.multiply(wacAtFrom.getOrDefault(key.itemId() + "_" + key.siteId(), ZERO))
                    : fifoOpeningGTMap.getOrDefault(key, ZERO);

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());

            // Tính tổng PS nhập / PS xuất trong kỳ
            BigDecimal slPsNhap = ZERO, gtPsNhap = ZERO;
            BigDecimal slPsXuat = ZERO, gtPsXuat = ZERO;

            List<StockCardRow> rows = new ArrayList<>();

            rows.add(StockCardRow.builder()
                    .transactionType(OPENING)
                    .runningQty(openingSL)
                    .runningAmount(openingGT)
                    .build());

            BigDecimal runningQty = openingSL;
            BigDecimal runningAmount = openingGT;

            for (Object[] tx : transactions) {
                // (item_id[0], site_id[1], action[2], command[3], qty[4], amount[5],
                //  header_id[6], code[7], description[8], trans_date[9])
                String command = (String) tx[3];
                BigDecimal qty = tx[4] != null ? (BigDecimal) tx[4] : ZERO;
                BigDecimal amount = tx[5] != null ? (BigDecimal) tx[5] : ZERO;
                boolean isIncrease = "INCREASE".equals(command);

                if (isIncrease) {
                    runningQty = runningQty.add(qty);
                    runningAmount = runningAmount.add(amount);
                    slPsNhap = slPsNhap.add(qty);
                    gtPsNhap = gtPsNhap.add(amount);
                } else {
                    runningQty = runningQty.subtract(qty);
                    runningAmount = runningAmount.subtract(amount);
                    slPsXuat = slPsXuat.add(qty);
                    gtPsXuat = gtPsXuat.add(amount);
                }

                Instant transDate = tx[9] instanceof Timestamp ts ? ts.toInstant()
                        : tx[9] instanceof Instant i ? i : null;

                rows.add(StockCardRow.builder()
                        .transDate(transDate)
                        .invHeaderCode((String) tx[7])
                        .description((String) tx[8])
                        .transactionType((String) tx[2])
                        .inboundQty(isIncrease ? qty : null)
                        .inboundAmount(isIncrease ? amount : null)
                        .outboundQty(isIncrease ? null : qty)
                        .outboundAmount(isIncrease ? null : amount)
                        .runningQty(runningQty)
                        .runningAmount(runningAmount)
                        .build());
            }

            result.add(StockCardResponse.builder()
                    .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                    .itemName(itemInfo != null ? itemInfo.getName() : null)
                    .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                    .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                    .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                    .siteCode(siteCodeMap.get(key.siteId()))
                    .siteName(siteNameMap.get(key.siteId()))
                    .slTonDau(openingSL)
                    .gtTonDau(openingGT)
                    .slPsNhap(slPsNhap)
                    .gtPsNhap(gtPsNhap)
                    .slPsXuat(slPsXuat)
                    .gtPsXuat(gtPsXuat)
                    .slTonCuoi(runningQty)
                    .gtTonCuoi(runningAmount)
                    .rows(rows)
                    .build());
        }

        result.sort(Comparator.comparing(StockCardResponse::getItemCode,
                Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StockCardResponse::getSiteCode,
                        Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private Map<String, BigDecimal> fetchAvgCost(Long companyId, Instant asOf,
                                                  List<Long> itemIds, List<Long> siteIds) {
        if (itemIds.isEmpty()) return Collections.emptyMap();
        boolean siteIdsEmpty = siteIds.isEmpty();
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;
        return itemSiteHistoryRepo.findLatestAverageCostsBefore(
                        companyId, asOf, itemIds, false, safeSiteIds, siteIdsEmpty
                ).stream()
                .filter(row -> row[0] != null && row[1] != null && row[2] != null)
                .collect(Collectors.toMap(
                        row -> ((Number) row[0]).longValue() + "_" + ((Number) row[1]).longValue(),
                        row -> (BigDecimal) row[2],
                        (a, b) -> a
                ));
    }
}
