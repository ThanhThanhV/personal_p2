package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.response.InventoryClosingStockResponse;
import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryClosingStockService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ItemWarehouseHistoryRepo itemWarehouseHistoryRepo;
    private final ItemSiteRepo itemSiteRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final InventoryReportService inventoryReportService;

    @Transactional(readOnly = true)
    public List<InventoryClosingStockResponse> report(Long companyId, InventoryReportFilter search) {
        List<Long> warehouseIds = resolveWarehouseCodes(companyId, search.getWarehouseCodes());
        List<Long> itemIds = resolveItemCodes(companyId, search.getItemCodes());

        List<String> periods = search.getPeriods();
        List<InventoryClosingStockResponse> result = new ArrayList<>();

        if (periods != null && periods.isEmpty()) return result;

        if (periods == null) {
            result.addAll(fetchClosingStock(companyId, itemIds, warehouseIds, Instant.now(), null));
        } else {
            for (String period : periods) {
                YearMonth ym = YearMonth.parse(period);
                Instant asOf = ym.plusMonths(1).atDay(1).atStartOfDay(VN_ZONE).toInstant();
                result.addAll(fetchClosingStock(companyId, itemIds, warehouseIds, asOf, period));
            }
        }

        return result;
    }

    private List<InventoryClosingStockResponse> fetchClosingStock(
            Long companyId,
            List<Long> itemIds,
            List<Long> warehouseIds,
            Instant asOf,
            String period
    ) {
        boolean itemIdsEmpty = itemIds == null || itemIds.isEmpty();
        boolean warehouseIdsEmpty = warehouseIds == null || warehouseIds.isEmpty();

        // Query 1: on_hand cuối kỳ per (item, site, warehouse) — dùng SUM(quantity by command)
        List<Object[]> onHandRows = itemWarehouseHistoryRepo.findOnHandSnapshotBefore(
                companyId,
                asOf,
                itemIdsEmpty ? List.of(0L) : itemIds,
                itemIdsEmpty,
                List.of(0L),  // siteIds: lấy tất cả site
                true,
                warehouseIdsEmpty ? List.of(0L) : warehouseIds,
                warehouseIdsEmpty
        );

        if (onHandRows.isEmpty()) return Collections.emptyList();

        // Collect unique itemIds và siteIds từ kết quả để batch query
        Set<Long> resultItemIds = new HashSet<>();
        Set<Long> resultSiteIds = new HashSet<>();
        for (Object[] row : onHandRows) {
            resultItemIds.add(((Number) row[0]).longValue());
            resultSiteIds.add(((Number) row[1]).longValue());
        }

        // Query 2: averageCost theo (item, site) từ item_site
        Map<String, BigDecimal> avgCostMap;
        try (Stream<ItemSite> stream = itemSiteRepo.findByCompanyIdAndItemIdInAndSiteIdIn(
                companyId, resultItemIds, resultSiteIds)) {
            avgCostMap = stream.collect(Collectors.toMap(
                    is -> is.getItemId() + "_" + is.getSiteId(),
                    is -> is.getAverageCost() != null ? is.getAverageCost() : BigDecimal.ZERO,
                    (a, b) -> a
            ));
        }

        // Master data (fetchItemInfoMap và fetchSiteNameMap được cache)
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = inventoryReportService.fetchWarehouseNameMap(companyId);
        Map<Long, String> warehouseCodeMap = fetchWarehouseCodeMap(companyId);
        Map<Long, String> siteCodeMap = fetchSiteCodeMap(companyId);

        List<InventoryClosingStockResponse> rows = new ArrayList<>(onHandRows.size());
        for (Object[] row : onHandRows) {
            Long itemId = ((Number) row[0]).longValue();
            Long siteId = ((Number) row[1]).longValue();
            Long warehouseId = ((Number) row[2]).longValue();
            BigDecimal slTonCuoi = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;

            BigDecimal avgCost = avgCostMap.getOrDefault(itemId + "_" + siteId, BigDecimal.ZERO);
            BigDecimal gtTonCuoi = slTonCuoi.multiply(avgCost);

            ItemInfo itemInfo = itemInfoMap.get(itemId);

            rows.add(InventoryClosingStockResponse.builder()
                    .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                    .itemName(itemInfo != null ? itemInfo.getName() : null)
                    .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                    .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                    .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                    .siteCode(siteCodeMap.get(siteId))
                    .siteName(siteNameMap.get(siteId))
                    .warehouseCode(warehouseCodeMap.get(warehouseId))
                    .warehouseName(warehouseNameMap.get(warehouseId))
                    .period(period)
                    .slTonCuoi(slTonCuoi)
                    .gtTonCuoi(gtTonCuoi)
                    .averageCost(avgCost)
                    .build());
        }

        return rows;
    }

    private List<Long> resolveWarehouseCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        try (Stream<Warehouse> stream = warehouseRepo.findByCompanyIdAndCodeIn(companyId, new HashSet<>(codes))) {
            return stream.map(Warehouse::getId).collect(Collectors.toList());
        }
    }

    private List<Long> resolveItemCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        return itemRepo.findByCompanyIdAndCodeIn(companyId, new HashSet<>(codes))
                .stream().map(Item::getId).collect(Collectors.toList());
    }

    private Map<Long, String> fetchWarehouseCodeMap(Long companyId) {
        return warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getId, Warehouse::getCode, (a, b) -> a));
    }

    private Map<Long, String> fetchSiteCodeMap(Long companyId) {
        return siteRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));
    }
}
