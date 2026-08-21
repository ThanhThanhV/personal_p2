package com.xdp.inv.report.closing_stock_v2.service;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.closing_stock_v2.dto.ClosingStockV2Request;
import com.xdp.inv.report.closing_stock_v2.dto.ClosingStockV2Response;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.lib.dto.RequestContext;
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
    private final ItemSiteRepo itemSiteRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final InventoryReportService inventoryReportService;

    record Key(Long itemId, Long siteId, Long warehouseId) {}

    @Transactional(readOnly = true)
    public List<ClosingStockV2Response> search(RequestContext ctx, ClosingStockV2Request request) {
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

        // 5. Period: history from fromInstant to toInstant (toDate inclusive → use next instant)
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

        // 7. Collect item/site ids for master data
        Set<Long> allItemIds = allKeys.stream().map(Key::itemId).collect(Collectors.toSet());
        Set<Long> allSiteIds = allKeys.stream().map(Key::siteId).collect(Collectors.toSet());

        // 8. Average cost from item_site (current)
        Map<String, BigDecimal> avgCostMap;
        try (Stream<ItemSite> stream = itemSiteRepo.findByCompanyIdAndItemIdInAndSiteIdIn(companyId, allItemIds, allSiteIds)) {
            avgCostMap = stream.collect(Collectors.toMap(
                    is -> is.getItemId() + "_" + is.getSiteId(),
                    is -> is.getAverageCost() != null ? is.getAverageCost() : BigDecimal.ZERO,
                    (a, b) -> a
            ));
        }

        // 9. Master data (cached)
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = inventoryReportService.fetchWarehouseNameMap(companyId);
        Map<Long, String> siteCodeMap = siteRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));
        Map<Long, String> warehouseCodeMap = warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getId, Warehouse::getCode, (a, b) -> a));

        // 10. Build result
        List<ClosingStockV2Response> result = new ArrayList<>(allKeys.size());
        for (Key key : allKeys) {
            BigDecimal opening = summaryMap.getOrDefault(key, BigDecimal.ZERO)
                    .add(gapMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal closing = opening.add(periodMap.getOrDefault(key, BigDecimal.ZERO));

            BigDecimal avgCost = avgCostMap.getOrDefault(key.itemId() + "_" + key.siteId(), BigDecimal.ZERO);
            BigDecimal gtTonCuoi = closing.multiply(avgCost);

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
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
