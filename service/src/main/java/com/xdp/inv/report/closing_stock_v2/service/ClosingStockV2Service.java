package com.xdp.inv.report.closing_stock_v2.service;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.closing_stock_v2.dto.ClosingStockV2Request;
import com.xdp.inv.report.closing_stock_v2.dto.ClosingStockV2Response;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClosingStockV2Service {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final ItemWarehouseHistoryRepo historyRepo;
    private final ItemSiteHistoryRepo itemSiteHistoryRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final InventoryReportService inventoryReportService;

    record Key(Long itemId, Long siteId, Long warehouseId) {}

    @Transactional(readOnly = true)
    public List<ClosingStockV2Response> search(RequestContext ctx, ClosingStockV2Request request) {
        if (request == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.closing_stock_v2_report_request_required);
        if (request.getFromDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.closing_stock_v2_report_from_date_required);
        if (request.getToDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.closing_stock_v2_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        // 1. Resolve filters — early exit if no site/item filter at all
        List<Long> siteIds = resolveSiteIds(companyId, request);
        List<Long> itemIds = resolveItemIds(companyId, request);

        boolean hasSiteFilter = !siteIds.isEmpty();
        boolean hasItemFilter = !itemIds.isEmpty();
        if (!hasSiteFilter && !hasItemFilter) return Collections.emptyList();

        // Resolve warehouse IDs: if warehouseIds provided → use them (ignore siteIds);
        // else if siteIds provided → expand to all warehouses in those sites
        List<Long> warehouseIds = resolveWarehouseIds(companyId, request, siteIds);

        boolean warehouseIdsEmpty = warehouseIds.isEmpty();
        boolean itemIdsEmpty = !hasItemFilter;
        List<Long> safeWarehouseIds = warehouseIdsEmpty ? List.of(0L) : warehouseIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        // 2. Find last closed month strictly before fromDate's month (in VN timezone)
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate lastClosedMonth = monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);

        // 3. Opening base from WarehouseMonthlySummary
        Map<Key, BigDecimal> summaryMap = new HashMap<>();
        Instant gapStart;

        if (lastClosedMonth != null) {
            List<WarehouseMonthlySummary> summaryRows = monthlySummaryRepo.findClosingByMonthWithFilters(
                    companyId, lastClosedMonth,
                    safeWarehouseIds, warehouseIdsEmpty,
                    safeItemIds, itemIdsEmpty
            );
            for (WarehouseMonthlySummary s : summaryRows) {
                Key key = new Key(s.getItemId(), s.getSiteId(), s.getWarehouseId());
                summaryMap.merge(key, s.getClosingQty() != null ? s.getClosingQty() : BigDecimal.ZERO, BigDecimal::add);
            }
            gapStart = lastClosedMonth.plusMonths(1).withDayOfMonth(1).atStartOfDay(VN_ZONE).toInstant();
        } else {
            gapStart = Instant.EPOCH;
        }

        // 4. Gap: history from gapStart to fromInstant (exclusive)
        Map<Key, BigDecimal> gapMap = new HashMap<>();
        if (gapStart.isBefore(fromInstant)) {
            gapMap = toNetQtyMap(historyRepo.findNetQtyInRange(
                    companyId, gapStart, fromInstant,
                    safeItemIds, itemIdsEmpty,
                    safeWarehouseIds, warehouseIdsEmpty
            ));
        }

        // 5. Period: history from fromInstant to toInstant (toDate inclusive)
        Map<Key, BigDecimal> periodMap = toNetQtyMap(historyRepo.findNetQtyInRange(
                companyId, fromInstant, toInstant,
                safeItemIds, itemIdsEmpty,
                safeWarehouseIds, warehouseIdsEmpty
        ));

        // 6. Merge all keys
        Set<Key> allKeys = new HashSet<>();
        allKeys.addAll(summaryMap.keySet());
        allKeys.addAll(gapMap.keySet());
        allKeys.addAll(periodMap.keySet());

        if (allKeys.isEmpty()) return Collections.emptyList();

        // 7. Master data
        Set<Long> allItemIds = allKeys.stream().map(Key::itemId).collect(Collectors.toSet());
        Set<Long> allSiteIds = allKeys.stream().map(Key::siteId).collect(Collectors.toSet());

        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = inventoryReportService.fetchWarehouseNameMap(companyId);
        Map<Long, String> siteCodeMap = siteRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));
        Map<Long, String> warehouseCodeMap = warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getId, Warehouse::getCode, (a, b) -> a));

        // 8. Split items by pricing method
        List<Long> averageItemIds = new ArrayList<>();
        List<Long> fifoItemIds = new ArrayList<>();
        for (Long id : allItemIds) {
            ItemInfo info = itemInfoMap.get(id);
            if (info != null && ApplicationConstants.PricingMethod.MOVING_AVERAGE.name().equals(info.getPricingMethod())) {
                averageItemIds.add(id);
            } else {
                fifoItemIds.add(id);
            }
        }

        // 9a. AVERAGE: WAC tại toInstant (không phải WAC hiện tại)
        Map<String, BigDecimal> avgCostAtToDate = fetchAvgCostAtToDate(companyId, toInstant, averageItemIds, new ArrayList<>(allSiteIds));

        // 9b. FIFO: net amount từ lot_history (command INCREASE/DECREASE) đến toInstant
        Map<Key, BigDecimal> fifoNetAmountMap = fetchFifoNetAmount(companyId, toInstant, fifoItemIds, warehouseIds);

        // 10. Build result
        List<ClosingStockV2Response> result = new ArrayList<>(allKeys.size());
        for (Key key : allKeys) {
            BigDecimal opening = summaryMap.getOrDefault(key, BigDecimal.ZERO)
                    .add(gapMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal closing = opening.add(periodMap.getOrDefault(key, BigDecimal.ZERO));

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            boolean isAverage = averageItemIds.contains(key.itemId());

            BigDecimal gtTonCuoi;
            BigDecimal avgCost;
            if (isAverage) {
                avgCost = avgCostAtToDate.getOrDefault(key.itemId() + "_" + key.siteId(), BigDecimal.ZERO);
                gtTonCuoi = closing.multiply(avgCost);
            } else {
                // FIFO: giá trị tồn = net amount từ toàn bộ lịch sử đến toInstant
                gtTonCuoi = fifoNetAmountMap.getOrDefault(key, BigDecimal.ZERO);
                avgCost = closing.compareTo(BigDecimal.ZERO) != 0
                        ? gtTonCuoi.divide(closing, 6, java.math.RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
            }

            result.add(ClosingStockV2Response.builder()
                    .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                    .itemName(itemInfo != null ? itemInfo.getName() : null)
                    .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                    .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                    .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                    .siteCode(siteCodeMap.get(key.siteId()))
                    .siteName(siteNameMap.get(key.siteId()))
                    .warehouseCode(warehouseCodeMap.get(key.warehouseId()))
                    .warehouseName(warehouseNameMap.get(key.warehouseId()))
                    .slTonCuoi(closing)
                    .gtTonCuoi(gtTonCuoi)
                    .averageCost(avgCost)
                    .build());
        }

        result.sort(Comparator.comparing(ClosingStockV2Response::getItemCode, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    /**
     * AVERAGE items: lấy WAC tại thời điểm toInstant từ item_site_history
     * (thay vì WAC hiện tại từ item_site để tránh sai khi query kỳ quá khứ)
     */
    private Map<String, BigDecimal> fetchAvgCostAtToDate(Long companyId, Instant toInstant,
                                                          List<Long> itemIds, List<Long> siteIds) {
        if (itemIds.isEmpty()) return Collections.emptyMap();
        boolean itemIdsEmpty = false;
        boolean siteIdsEmpty = siteIds.isEmpty();
        List<Long> safeItemIds = itemIds;
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;

        return itemSiteHistoryRepo.findLatestAverageCostsBefore(
                        companyId, toInstant,
                        safeItemIds, itemIdsEmpty,
                        safeSiteIds, siteIdsEmpty
                ).stream()
                .filter(row -> row[0] != null && row[1] != null && row[2] != null)
                .collect(Collectors.toMap(
                        row -> ((Number) row[0]).longValue() + "_" + ((Number) row[1]).longValue(),
                        row -> (BigDecimal) row[2],
                        (a, b) -> a
                ));
    }

    /**
     * FIFO items: tính giá trị tồn cuối = SUM(INCREASE amounts) - SUM(DECREASE amounts) từ lot_history.
     * lot_history.command (INCREASE/DECREASE) phản ánh đúng chiều tác động đến tồn kho cho mọi loại phiếu
     * (GR, GI, ADJ-IN, ADJ-OUT, TRN, SPLIT, MERGE) — không cần phân loại theo transaction code.
     */
    private Map<Key, BigDecimal> fetchFifoNetAmount(Long companyId, Instant toInstant,
                                                     List<Long> fifoItemIds, List<Long> warehouseIds) {
        if (fifoItemIds.isEmpty()) return Collections.emptyMap();
        boolean itemIdsEmpty = false;
        boolean warehouseIdsEmpty = warehouseIds.isEmpty();
        List<Long> safeWarehouseIds = warehouseIdsEmpty ? List.of(0L) : warehouseIds;

        List<Object[]> rows = historyRepo.findNetAmountUpTo(
                companyId, toInstant,
                fifoItemIds, itemIdsEmpty,
                safeWarehouseIds, warehouseIdsEmpty
        );

        Map<Key, BigDecimal> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            Key key = new Key(
                    ((Number) row[0]).longValue(),
                    ((Number) row[1]).longValue(),
                    ((Number) row[2]).longValue()
            );
            BigDecimal amount = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;
            map.put(key, amount);
        }
        return map;
    }

    private Map<Key, BigDecimal> toNetQtyMap(List<Object[]> rows) {
        Map<Key, BigDecimal> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            Key key = new Key(
                    ((Number) row[0]).longValue(),
                    ((Number) row[1]).longValue(),
                    ((Number) row[2]).longValue()
            );
            BigDecimal qty = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;
            map.merge(key, qty, BigDecimal::add);
        }
        return map;
    }

    private List<Long> resolveSiteIds(Long companyId, ClosingStockV2Request request) {
        List<Long> ids = new ArrayList<>();
        if (request.getSiteIds() != null) ids.addAll(request.getSiteIds());
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            siteRepo.findByCompanyId(companyId).stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(Site::getId)
                    .forEach(ids::add);
        }
        return ids.stream().distinct().collect(Collectors.toList());
    }

    private List<Long> resolveWarehouseIds(Long companyId, ClosingStockV2Request request, List<Long> siteIds) {
        List<Long> ids = new ArrayList<>();
        if (request.getWarehouseIds() != null) ids.addAll(request.getWarehouseIds());
        if (request.getWarehouseCodes() != null && !request.getWarehouseCodes().isEmpty()) {
            try (Stream<Warehouse> stream = warehouseRepo.findByCompanyIdAndCodeIn(
                    companyId, new HashSet<>(request.getWarehouseCodes()))) {
                stream.map(Warehouse::getId).forEach(ids::add);
            }
        }
        ids = ids.stream().distinct().collect(Collectors.toList());

        // If no explicit warehouse filter but siteIds provided → expand to all warehouses in those sites
        if (ids.isEmpty() && !siteIds.isEmpty()) {
            try (Stream<Warehouse> stream = warehouseRepo.findByCompanyIdAndSiteIdInAndStatus(
                    companyId, siteIds, 1)) {
                stream.map(Warehouse::getId).forEach(ids::add);
            }
        }
        return ids;
    }

    private List<Long> resolveItemIds(Long companyId, ClosingStockV2Request request) {
        List<Long> ids = new ArrayList<>();
        if (request.getItemIds() != null) ids.addAll(request.getItemIds());
        if (request.getItemCodes() != null && !request.getItemCodes().isEmpty()) {
            itemRepo.findByCompanyIdAndCodeIn(companyId, new HashSet<>(request.getItemCodes()))
                    .stream().map(Item::getId).forEach(ids::add);
        }
        return ids.stream().distinct().collect(Collectors.toList());
    }
}
